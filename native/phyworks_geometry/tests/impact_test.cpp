#include "impact.hpp"
#include <iostream>
#include <limits>

namespace {
constexpr double pi=3.14159265358979323846;
void require(bool value){if(!value)throw std::runtime_error("Local impact energy assertion failed");}
std::array<double,13> input(int kind,double energy,double thickness,bool through){
    const std::array<std::array<double,6>,5> materials{{
        {1000,.01,.01,10,2000,1000},{700,20,4,250,1600,1000},{2400,30,3,100,880,1800},
        {2500,50,40,8,800,1700},{7800,250,400,50000,490,1800}}};
    const auto& m=materials[kind];
    return {static_cast<double>(kind),m[0],m[1],m[2],m[3],m[4],m[5],.009,thickness,energy,1000,.5,through?1.:0.};
}
double volume(const std::array<double,13>& i,const std::array<double,14>& p){
    double r=p[1];
    if(p[0]<i[8])return pi*r*r*p[0]/3;
    return pi*r*r*p[0]+pi*p[3]*(p[2]*p[2]+r*p[2]-2*r*r)/3;
}
void accounting(const std::array<double,13>& i,const std::array<double,14>& p){
    for(double value:p)require(std::isfinite(value)&&value>=0);
    double spent=p[6]+p[10]+p[11]+p[12]+p[13],removed=volume(i,p);
    require(spent<=i[9]+std::max(1e-12,i[9]*1e-12));require(p[0]<=i[8]&&p[4]<=.25);
    require(std::abs(p[11]-removed*i[2]*1e6)<=std::max(1e-12,p[11]*1e-10));
    require(p[5]<=i[1]*removed+1e-12&&p[6]<=.5*p[5]*80*80+1e-12);
    require(p[7]<=i[6]+1e-9);
    require(std::abs(i[1]*removed*i[5]*(p[7]-293)-p[13])<=std::max(1e-9,p[13]*1e-9));
    if(p[9]==0)require(p[10]==0);
}
}
int main(){
    for(int kind=0;kind<5;kind++)for(double energy:{0.,.001,.1,1.,25.,100.,1000.,1e9})
        for(double thickness:{1e-6,.003,.05,64.})for(bool through:{false,true}){
            auto i=input(kind,energy,thickness,through);auto p=phyworks::local_impact(i);accounting(i,p);
            if(energy==0)require(p[0]==0&&p[5]==0&&p[9]==0);
            if(kind==0)require(p[5]==0&&p[6]==0&&p[8]==0&&p[9]==0&&p[10]==0);
        }
    auto stone=input(2,100,.05,false);auto crater=phyworks::local_impact(stone);
    require(crater[1]>.0045&&crater[0]<.01&&std::abs(crater[11]-50)<1e-10);
    auto glass=input(3,1,.003,false);auto small=phyworks::local_impact(glass);
    require(small[9]==1&&small[4]>0&&small[4]<.02);
    auto insufficient=input(3,5,.003,true);auto partial=phyworks::local_impact(insufficient);
    require(partial[0]<.003&&partial[2]==0&&partial[3]==0);
    bool rejected=false;glass[0]=.5;
    try{phyworks::local_impact(glass);}catch(const std::invalid_argument&){rejected=true;}require(rejected);
    std::cout<<"PHYWORKS_LOCAL_IMPACT_PASS ledger, cutter volume, local glass, underfunded penetration, bounds\n";
}
