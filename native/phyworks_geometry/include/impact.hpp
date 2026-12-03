#pragma once
#include <array>
#include <algorithm>
#include <cmath>
#include <stdexcept>

namespace phyworks {
// Axisymmetric cohesive cells preserve contact resolution without persistent state.
inline std::array<double,2> impact_cohesive(double radius,double budget,double work_per_area){
    constexpr double pi=3.14159265358979323846;
    constexpr int cells=32;
    if(budget==0)return {0,0};
    double maximum=std::min(.25,std::max(std::min(radius,.25),std::sqrt(budget/(pi*work_per_area))));
    double core=std::min(maximum,radius*.25),decay=std::max(radius,maximum*.2),total=0;
    auto ring=[&](int cell){return core*std::pow(maximum/core,static_cast<double>(cell)/(cells-1));};
    for(int cell=0;cell<cells;cell++){
        double inner=cell==0?0:ring(cell-1),outer=ring(cell);
        double middle=cell==0?0:std::sqrt((inner*inner+outer*outer)*.5);
        total+=pi*(outer*outer-inner*inner)*std::exp(-middle/decay);
    }
    double failed=0,spent=0;
    for(int cell=0;cell<cells;cell++){
        double inner=cell==0?0:ring(cell-1),outer=ring(cell);
        double middle=cell==0?0:std::sqrt((inner*inner+outer*outer)*.5),area=pi*(outer*outer-inner*inner);
        double local=budget*area*std::exp(-middle/decay)/total,cost=area*work_per_area;
        if(local>=cost){failed=std::min(.25,outer);spent+=cost;}
    }
    return {failed,std::min(budget,spent)};
}

// Geometry, cohesive work, ejecta, heat and further structural work share one ledger.
inline std::array<double,14> local_impact(const std::array<double,13>& p){
    constexpr double pi=3.14159265358979323846,ambient=293;
    for(double value:p)if(!std::isfinite(value)||value<0||value>1e9)throw std::invalid_argument("Invalid local impact input");
    if(p[0]>4||std::floor(p[0])!=p[0]||p[1]<1e-9||p[2]<1e-9||p[3]<1e-9||p[4]<1e-9||p[5]<1e-9||p[6]<294
            ||p[7]<1e-6||p[7]>1||p[8]<1e-6||p[8]>64||p[11]>1||(p[12]!=0&&p[12]!=1))
        throw std::invalid_argument("Invalid local impact range");
    double energy=p[9],radius=p[7]*.5,area=pi*radius*radius,yield=p[2]*1e6;
    if(energy==0)return {0,radius,0,0,0,0,0,ambient,0,0,0,0,0,0};
    bool soft=p[0]==0,brittle=p[0]==2||p[0]==3,metal=p[0]==4;
    double desired_spall_depth=std::min(p[8]*.35,std::max(p[7]*.25,1e-6));
    double cohesive_budget=soft?0:energy*(brittle?.35:metal?.08:.22);
    double cohesive_per_area=p[4]+p[3]*1e6*desired_spall_depth*.01;
    auto failure=impact_cohesive(radius,cohesive_budget,cohesive_per_area);
    double failed_radius=failure[0],cohesive_work=failure[1],remaining=std::max(0.,energy-cohesive_work);
    double geometry_budget=std::min(remaining,energy*(soft?.7:metal?.55:.5));
    double entry=radius,exit=radius,spall_depth=0,depth,volume;
    double through_work=yield*area*p[8];
    if(p[12]!=0&&geometry_budget>=through_work){
        depth=p[8];volume=area*depth;
        if(!soft&&!metal&&failed_radius>radius){
            double extra_volume=std::max(0.,geometry_budget/yield-volume);
            double q=3*extra_volume/(pi*desired_spall_depth);
            exit=std::min(failed_radius,(std::sqrt(9*radius*radius+4*q)-radius)*.5);
            exit=std::max(radius,exit);
            if(exit>radius){
                spall_depth=desired_spall_depth;
                volume+=pi*spall_depth*(exit*exit+exit*radius-2*radius*radius)/3;
            }
        }
    }else{
        entry=std::max(radius,std::min(failed_radius,radius*3));exit=0;
        double cone_area=pi*entry*entry/3;
        depth=std::min(p[8]*.95,geometry_budget/(yield*cone_area));
        volume=cone_area*depth;
    }
    double geometry_work=std::min(geometry_budget,yield*volume);remaining=std::max(0.,remaining-geometry_work);
    double affected_mass=volume*p[1],mass=soft?0:affected_mass*(metal?.25:.65);
    double ejecta=soft?0:std::min(remaining,std::min(energy*(brittle?.12:metal?.025:.08),.5*mass*80*80));
    remaining=std::max(0.,remaining-ejecta);
    double heat=ambient,heat_work=0,heat_capacity=affected_mass*p[5];
    if(!soft&&heat_capacity>0){
        heat_work=std::min(remaining,std::min(energy*(metal?.25:.04),heat_capacity*(p[6]-ambient)));
        heat+=heat_work/heat_capacity;remaining=std::max(0.,remaining-heat_work);
    }
    double rim=0;
    if(metal&&volume>0){
        double displaced_volume=volume*(1-.25),rim_width=radius*.25;
        rim=std::min(radius*.3,displaced_volume/(pi*radius*rim_width))*p[11];
    }
    bool failed=cohesive_work>0;
    return {depth,entry,exit,spall_depth,failed_radius,mass,ejecta,heat,rim,failed?1.:0.,failed?remaining:0,geometry_work,cohesive_work,heat_work};
}
}
