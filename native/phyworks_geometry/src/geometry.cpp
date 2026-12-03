#include "geometry.hpp"
#include <algorithm>
#include <cmath>
#include <limits>
#include <numeric>
#include <stdexcept>

namespace phyworks {
namespace {
constexpr double epsilon = 1e-7;
Vec3 sub(Vec3 a, Vec3 b) { return {a.x-b.x,a.y-b.y,a.z-b.z}; }
Vec3 cross(Vec3 a, Vec3 b) { return {a.y*b.z-a.z*b.y,a.z*b.x-a.x*b.z,a.x*b.y-a.y*b.x}; }
double dot(Vec3 a, Vec3 b) { return a.x*b.x+a.y*b.y+a.z*b.z; }
double axis(Vec3 a, int i) { return i==0?a.x:i==1?a.y:a.z; }
Bounds combine(Bounds a, Bounds b) {
    return {{std::min(a.min.x,b.min.x),std::min(a.min.y,b.min.y),std::min(a.min.z,b.min.z)},
            {std::max(a.max.x,b.max.x),std::max(a.max.y,b.max.y),std::max(a.max.z,b.max.z)}};
}
bool interval(const Bounds& bounds, const Ray& ray, double& low, double& high) {
    low=0;high=ray.limit;
    for(int i=0;i<3;++i) {
        double origin=axis(ray.start,i),dir=axis(ray.direction,i),min=axis(bounds.min,i),max=axis(bounds.max,i);
        if(std::abs(dir)<1e-12) { if(origin<min-epsilon||origin>max+epsilon)return false; }
        else {
            double a=(min-origin)/dir,b=(max-origin)/dir;
            if(a>b)std::swap(a,b);
            low=std::max(low,a);high=std::min(high,b);
            if(low>high+epsilon)return false;
        }
    }
    return high>=0;
}
bool finite(Vec3 v) { return std::isfinite(v.x)&&std::isfinite(v.y)&&std::isfinite(v.z); }
double bounds_distance(const Bounds& bounds, Vec3 point) {
    double result = 0;
    for (int i = 0; i < 3; ++i) {
        double value = axis(point, i);
        double delta = value - std::clamp(value, axis(bounds.min, i), axis(bounds.max, i));
        result += delta * delta;
    }
    return result;
}

// Closest point on a non-degenerate triangle, expressed in barycentric coordinates.
std::array<double, 3> closest(Vec3 p, Vec3 a, Vec3 b, Vec3 c) {
    Vec3 ab = sub(b, a), ac = sub(c, a), ap = sub(p, a);
    double d1 = dot(ab, ap), d2 = dot(ac, ap);
    if (d1 <= 0 && d2 <= 0) return {1, 0, 0};
    Vec3 bp = sub(p, b);
    double d3 = dot(ab, bp), d4 = dot(ac, bp);
    if (d3 >= 0 && d4 <= d3) return {0, 1, 0};
    double vc = d1*d4 - d3*d2;
    if (vc <= 0 && d1 >= 0 && d3 <= 0) { double v = d1/(d1-d3); return {1-v, v, 0}; }
    Vec3 cp = sub(p, c);
    double d5 = dot(ab, cp), d6 = dot(ac, cp);
    if (d6 >= 0 && d5 <= d6) return {0, 0, 1};
    double vb = d5*d2 - d1*d6;
    if (vb <= 0 && d2 >= 0 && d6 <= 0) { double w = d2/(d2-d6); return {1-w, 0, w}; }
    double va = d3*d6 - d5*d4;
    if (va <= 0 && d4-d3 >= 0 && d5-d6 >= 0) {
        double w = (d4-d3)/((d4-d3)+(d5-d6)); return {0, 1-w, w};
    }
    double inverse = 1/(va+vb+vc), v = vb*inverse, w = vc*inverse;
    return {1-v-w, v, w};
}
}

Geometry Geometry::mesh(std::vector<float> vertices, std::vector<int32_t> indices) {
    if(vertices.size()<9||vertices.size()%3||vertices.size()>6000000||indices.empty()||indices.size()%3||indices.size()>6000000)
        throw std::invalid_argument("Invalid or oversized triangle mesh");
    for(float value:vertices)if(!std::isfinite(value)||std::abs(value)>1000000)throw std::invalid_argument("Invalid mesh coordinate");
    for(int32_t index:indices)if(index<0||static_cast<size_t>(index)>=vertices.size()/3)throw std::invalid_argument("Invalid mesh index");
    Geometry result;result.vertices_=std::move(vertices);result.indices_=std::move(indices);
    for(size_t i=0;i<result.indices_.size();i+=3) {
        Bounds bounds{{1e30,1e30,1e30},{-1e30,-1e30,-1e30}};
        for(int j=0;j<3;++j) {
            size_t p=static_cast<size_t>(result.indices_[i+j])*3;
            Vec3 v{result.vertices_[p],result.vertices_[p+1],result.vertices_[p+2]};
            bounds=combine(bounds,{v,v});
        }
        result.bounds_.push_back(bounds);
    }
    result.order_.resize(result.bounds_.size());std::iota(result.order_.begin(),result.order_.end(),0);
    result.build(0,static_cast<uint32_t>(result.order_.size()));return result;
}

Geometry Geometry::boxes(std::vector<float> values) {
    if(values.empty()||values.size()%6||values.size()>4096*6)throw std::invalid_argument("Invalid box compound");
    Geometry result;result.boxes_=true;
    for(size_t i=0;i<values.size();i+=6) {
        Bounds bounds{{values[i],values[i+1],values[i+2]},{values[i+3],values[i+4],values[i+5]}};
        if(!finite(bounds.min)||!finite(bounds.max))throw std::invalid_argument("Invalid box coordinate");
        for(int j=0;j<3;++j)if(axis(bounds.min,j)>=axis(bounds.max,j)||std::abs(axis(bounds.min,j))>1000000||std::abs(axis(bounds.max,j))>1000000)
            throw std::invalid_argument("Invalid box bounds");
        result.bounds_.push_back(bounds);
    }
    result.order_.resize(result.bounds_.size());std::iota(result.order_.begin(),result.order_.end(),0);
    result.build(0,static_cast<uint32_t>(result.order_.size()));return result;
}

uint32_t Geometry::build(uint32_t begin,uint32_t count) {
    uint32_t index=static_cast<uint32_t>(nodes_.size());
    Bounds bounds=bounds_[order_[begin]];
    for(uint32_t i=begin+1;i<begin+count;++i)bounds=combine(bounds,bounds_[order_[i]]);
    nodes_.push_back({bounds,begin,count,0,0});
    if(count<=8)return index;
    Vec3 extent=sub(bounds.max,bounds.min);int split=extent.x>extent.y?0:1;if(axis(extent,split)<extent.z)split=2;
    uint32_t middle=begin+count/2;
    std::nth_element(order_.begin()+begin,order_.begin()+middle,order_.begin()+begin+count,[&](uint32_t a,uint32_t b){
        return axis(bounds_[a].min,split)+axis(bounds_[a].max,split)<axis(bounds_[b].min,split)+axis(bounds_[b].max,split);
    });
    uint32_t left=build(begin,middle-begin),right=build(middle,begin+count-middle);
    nodes_[index]={bounds,begin,0,left,right};return index;
}

double Geometry::mesh_exit(uint32_t nodeIndex,const Ray& ray,double best) const {
    const Node& node=nodes_[nodeIndex];double low,high;
    if(!interval(node.bounds,ray,low,high)||low>best)return best;
    if(!node.count)return mesh_exit(node.right,ray,mesh_exit(node.left,ray,best));
    for(uint32_t i=node.begin;i<node.begin+node.count;++i) {
        size_t triangle=static_cast<size_t>(order_[i])*3;
        auto vertex=[&](int j){size_t p=static_cast<size_t>(indices_[triangle+j])*3;return Vec3{vertices_[p],vertices_[p+1],vertices_[p+2]};};
        Vec3 a=vertex(0),e1=sub(vertex(1),a),e2=sub(vertex(2),a);
        Vec3 normal=cross(e1,e2);
        if(dot(normal,ray.direction)<=1e-14)continue;
        Vec3 p=cross(ray.direction,e2);double determinant=dot(e1,p);
        if(std::abs(determinant)<1e-14)continue;
        Vec3 t=sub(ray.start,a);double u=dot(t,p)/determinant;
        if(u<-epsilon||u>1+epsilon)continue;
        Vec3 q=cross(t,e1);double v=dot(ray.direction,q)/determinant;
        if(v<-epsilon||u+v>1+epsilon)continue;
        double distance=dot(e2,q)/determinant;
        if(distance>epsilon&&distance<=ray.limit&&distance<best)best=distance;
    }
    return best;
}

void Geometry::mesh_raycast(uint32_t nodeIndex,const Ray& ray,Contact& best) const {
    const Node& node=nodes_[nodeIndex];double low,high;
    if(!interval(node.bounds,ray,low,high)||low>best.distance)return;
    if(!node.count){mesh_raycast(node.left,ray,best);mesh_raycast(node.right,ray,best);return;}
    for(uint32_t i=node.begin;i<node.begin+node.count;++i){
        size_t triangle=static_cast<size_t>(order_[i])*3;
        auto vertex=[&](int j){size_t p=static_cast<size_t>(indices_[triangle+j])*3;return Vec3{vertices_[p],vertices_[p+1],vertices_[p+2]};};
        Vec3 a=vertex(0),e1=sub(vertex(1),a),e2=sub(vertex(2),a),normal=cross(e1,e2);
        if(dot(normal,ray.direction)>=-1e-14)continue;
        Vec3 p=cross(ray.direction,e2);double determinant=dot(e1,p);
        if(std::abs(determinant)<1e-14)continue;
        Vec3 t=sub(ray.start,a);double u=dot(t,p)/determinant;
        if(u<-epsilon||u>1+epsilon)continue;
        Vec3 q=cross(t,e1);double v=dot(ray.direction,q)/determinant;
        if(v<-epsilon||u+v>1+epsilon)continue;
        double distance=dot(e2,q)/determinant;
        if(distance<0||distance>ray.limit||distance>=best.distance)continue;
        double length=std::sqrt(dot(normal,normal));
        best={{ray.start.x+ray.direction.x*distance,ray.start.y+ray.direction.y*distance,ray.start.z+ray.direction.z*distance},
              {normal.x/length,normal.y/length,normal.z/length},distance};
    }
}

Contact Geometry::raycast(const Ray& ray) const {
    if(boxes_)throw std::invalid_argument("Exact surface raycast requires triangle geometry");
    if(!finite(ray.start)||!finite(ray.direction)||!std::isfinite(ray.limit)||ray.limit<=0||ray.limit>64
            ||std::abs(dot(ray.direction,ray.direction)-1)>1e-5
            ||std::max({std::abs(ray.start.x),std::abs(ray.start.y),std::abs(ray.start.z)})>1000000)
        throw std::invalid_argument("Invalid surface ray");
    Contact result;mesh_raycast(0,ray,result);return result;
}

void Geometry::box_intervals(uint32_t nodeIndex,const Ray& ray,std::vector<std::array<double,2>>& intervals) const {
    const Node& node=nodes_[nodeIndex];double low,high;
    if(!interval(node.bounds,ray,low,high))return;
    if(!node.count) {box_intervals(node.left,ray,intervals);box_intervals(node.right,ray,intervals);return;}
    for(uint32_t i=node.begin;i<node.begin+node.count;++i)
        if(interval(bounds_[order_[i]],ray,low,high))intervals.push_back({low,high});
}

double Geometry::exit_distance(const Ray& ray) const {
    if(!finite(ray.start)||!finite(ray.direction)||!std::isfinite(ray.limit)||ray.limit<=0||ray.limit>64||std::abs(dot(ray.direction,ray.direction)-1)>1e-5)
        throw std::invalid_argument("Invalid thickness ray");
    if(!boxes_)return mesh_exit(0,ray,std::numeric_limits<double>::infinity());
    std::vector<std::array<double,2>> intervals;intervals.reserve(32);box_intervals(0,ray,intervals);
    std::sort(intervals.begin(),intervals.end());
    if(intervals.empty()||intervals[0][0]>epsilon)return std::numeric_limits<double>::infinity();
    double end=intervals[0][1];
    for(size_t i=1;i<intervals.size()&&intervals[i][0]<=end+epsilon;++i)end=std::max(end,intervals[i][1]);
    return end<ray.limit-epsilon&&end>epsilon?end:std::numeric_limits<double>::infinity();
}

void Geometry::nearest(uint32_t node_index, Vec3 point, Vec3 normal, Projection& best, double& alignment) const {
    const Node& node = nodes_[node_index];
    constexpr double tie = 1e-14;
    if (bounds_distance(node.bounds, point) > best.distance_squared + tie) return;
    if (!node.count) {
        uint32_t first = node.left, second = node.right;
        if (bounds_distance(nodes_[first].bounds, point) > bounds_distance(nodes_[second].bounds, point))
            std::swap(first, second);
        nearest(first, point, normal, best, alignment);
        nearest(second, point, normal, best, alignment);
        return;
    }
    for (uint32_t i = node.begin; i < node.begin + node.count; ++i) {
        int32_t triangle = static_cast<int32_t>(order_[i]);
        auto vertex = [&](int corner) { size_t p = static_cast<size_t>(indices_[triangle*3+corner])*3;
            return Vec3{vertices_[p], vertices_[p+1], vertices_[p+2]}; };
        Vec3 a = vertex(0), b = vertex(1), c = vertex(2), n = cross(sub(b, a), sub(c, a));
        double norm = dot(n, n);
        if (norm < 1e-28) continue;
        auto w = closest(point, a, b, c);
        Vec3 delta{a.x*w[0]+b.x*w[1]+c.x*w[2]-point.x,
                   a.y*w[0]+b.y*w[1]+c.y*w[2]-point.y,
                   a.z*w[0]+b.z*w[1]+c.z*w[2]-point.z};
        double distance = dot(delta, delta), facing = dot(n, normal)/std::sqrt(norm);
        bool equal = std::abs(distance-best.distance_squared) <= tie;
        if (distance < best.distance_squared-tie || (equal && (facing > alignment+1e-10
                || (std::abs(facing-alignment) <= 1e-10 && triangle < best.triangle)))) {
            best = {triangle, distance, w}; alignment = facing;
        }
    }
}

Projection Geometry::project(Vec3 point, Vec3 preferred_normal) const {
    if (boxes_ || !finite(point) || !finite(preferred_normal)
            || std::max({std::abs(point.x), std::abs(point.y), std::abs(point.z)}) > 1000000
            || dot(preferred_normal, preferred_normal) > 1.00001)
        throw std::invalid_argument("Invalid surface projection query");
    Projection result; result.distance_squared = std::numeric_limits<double>::infinity();
    double alignment = -2;
    nearest(0, point, preferred_normal, result, alignment);
    if (result.triangle < 0) throw std::invalid_argument("Source has no non-degenerate surface triangle");
    return result;
}
}
